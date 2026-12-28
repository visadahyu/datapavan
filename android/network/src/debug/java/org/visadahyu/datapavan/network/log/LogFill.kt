package org.visadahyu.datapavan.network.log

import android.content.Context
import android.os.SystemClock
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.LocalDate
import java.time.ZoneId
import kotlin.concurrent.thread
import kotlinx.coroutines.runBlocking
import org.visadahyu.datapavan.network.NowActivity
import org.visadahyu.datapavan.network.activity.PastDays
import org.visadahyu.datapavan.network.activity.PastReader
import org.visadahyu.datapavan.network.blocking.BlockingSettings
import org.visadahyu.datapavan.network.blocking.BlockingState
import org.visadahyu.datapavan.network.summary.NoticeMarks
import org.visadahyu.datapavan.network.ui.BlockingView

/**
 * Debug builds only (scripts/verify-sends.sh): made-up days for the connection log, so that a check can ask what an app's history and
 * "Now" say of today beside days that nobody waited for (ADR 0061, decision 4). They go into the log the way the engine's records and
 * the days' own rows do, are sealed under the same keys, and go with them.
 */
object LogFill {
    /** What an app sent in one state to one [name], empty for a place whose name no connection said. */
    internal data class Send(val uid: Int, val bytes: Long, val state: Int, val name: String)

    /** The rows of one batch: below what the engine hands over at once. */
    private const val BATCH = 2_000

    /** An address of TEST-NET-1, which no traffic of a run has. */
    private val ADDRESS = byteArrayOf(192.toByte(), 0, 2, 1)

    /** How far `log-fill` is. */
    @Volatile
    private var filled = "log-fill idle"

    /** How the last `log-days-time` went. */
    @Volatile
    private var timed = "log-days-time idle"

    private val STATES = mapOf(
        "background" to AppState.BACKGROUND, "notification" to AppState.NOTIFICATION, "in-use" to AppState.IN_USE, "none" to AppState.NOT_TOLD,
    )

    /**
     * `log-sends DAY HOURS [UID:BYTES:STATE:NAME]...` puts so many whole hours of the network part into [log]'s DAY (days since 1970), and what each
     * app sent on it, `-` for no name; `log-fill ROWS UID` begins to spread so many flows of an app over the 29 days before today, or with `today`
     * behind it to put them all into today, which takes longer than a dump may, and `log-fill-result` says how far it is. `log-days-time` begins to
     * read the days as the opt-in notice does, holding none of them, and then as "Now" does, at once and a minute later;
     * `log-days-time-result` says how long each took. Says what it did, or null where [args] ask for none of them.
     */
    fun answer(context: Context, log: ConnectionLog, args: List<String>): String? = when {
        "log-sends" in args -> {
            val of = args.drop(args.indexOf("log-sends") + 1)
            val day = of.getOrNull(0)?.toLongOrNull()
            val hours = of.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..24 }
            val sends = of.drop(2).map(::sendOf)
            if (day == null || hours == null || null in sends) {
                "log-sends not understood"
            } else {
                put(log, day, hours, sends.filterNotNull())
                "log-sends $day hours $hours sends ${sends.size}"
            }
        }
        "log-fill" in args -> {
            val of = args.drop(args.indexOf("log-fill") + 1)
            val rows = of.getOrNull(0)?.toIntOrNull()
            val uid = of.getOrNull(1)?.toIntOrNull()
            if (rows == null || uid == null) {
                "log-fill not understood"
            } else {
                filled = "log-fill running"
                thread(name = "network-log-fill") { filled = fill(log, rows, uid, of.getOrNull(2) == "today") }
                "log-fill started"
            }
        }
        "log-fill-result" in args -> filled
        "log-days-time" in args -> {
            timed = "log-days-time running"
            thread(name = "network-log-time") { timed = time(context.applicationContext) }
            "log-days-time started"
        }
        "log-days-time-result" in args -> timed
        else -> null
    }

    internal fun sendOf(word: String): Send? {
        val parts = word.split(":", limit = 4).takeIf { it.size == 4 } ?: return null
        return Send(parts[0].toIntOrNull() ?: return null, parts[1].toLongOrNull() ?: return null, STATES[parts[2]] ?: return null, parts[3].takeIf { it != "-" }.orEmpty())
    }

    private fun put(log: ConnectionLog, day: Long, hours: Int, sends: List<Send>) {
        if (sends.isNotEmpty()) log.write(batch(sends.map { record(it, noon(day)) }))
        val rows = List(hours) { HeldRow(day, DayRecord.Hour.bytes(), forComparing = true) }
        log.last(object : HeldRows {
            override fun due() = rows
            override fun written() = Unit
            override fun forget() = Unit
        })
        log.settle()
    }

    private fun fill(log: ConnectionLog, rows: Int, uid: Int, intoToday: Boolean): String {
        val today = log.today()
        val days = if (intoToday) today..today else today - 29 until today
        val each = rows / days.count()
        for (day in days) {
            val at = noon(day)
            for (part in (0 until each).chunked(BATCH)) {
                // Two hundred names, as a phone's day has some hundreds, and none of them a tracker's.
                log.write(batch(part.map { record(Send(uid, 1_000, AppState.BACKGROUND, "place-${it % 200}.example"), at + it) }))
            }
            log.settle(60)
        }
        return "log-fill done rows ${each * days.count()} failures ${log.failures}"
    }

    /**
     * Every day kept, read once by a reader that had read none: in milliseconds, with whether there were days to compare. Then as "Now" asks for them:
     * once more by a reader that had read none, and by the same one when a minute has passed.
     */
    private fun time(context: Context): String {
        val began = SystemClock.elapsedRealtime()
        val look = PastReader(context, { NowActivity.trackerList() }, { NowActivity.groupOf(context.packageManager, it) }, PastDays(SystemClock::elapsedRealtime))
            .use { it.forNotice(Long.MIN_VALUE) }
        val found = when (look) {
            NoticeMarks.Look.None -> "none"
            NoticeMarks.Look.Closed -> "closed"
            is NoticeMarks.Look.Days -> "days"
        }
        val once = SystemClock.elapsedRealtime() - began
        var ahead = 0L
        val blocking = BlockingView(BlockingSettings.of(context).on, BlockingState.facts.value)
        val held = PastDays { SystemClock.elapsedRealtime() + ahead }
        val now = PastReader(context, { NowActivity.trackerList() }, { NowActivity.groupOf(context.packageManager, it) }, held).use { reader ->
            List(2) {
                val from = SystemClock.elapsedRealtime()
                runBlocking { reader.marked({ false }, blocking) }
                ahead += PastDays.FRESH_MS
                SystemClock.elapsedRealtime() - from
            }
        }
        // How many days it held in the end: a look that came to nothing is no fast one.
        return "log-days-time done $found $once now ${now[0]} next ${now[1]} held ${held.size}"
    }

    private fun noon(day: Long): Long = LocalDate.ofEpochDay(day).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** Records as the engine hands them over (core/net/src/log.rs). */
    internal fun batch(records: List<ByteArray>): ByteArray =
        ByteBuffer.allocate(4 + records.sumOf { 2 + it.size }).order(ByteOrder.LITTLE_ENDIAN).putInt(records.size)
            .apply { for (record in records) putShort(record.size.toShort()).put(record) }.array()

    /** A TCP flow of a second at [at], its name, if it has one, said by its own hello. */
    internal fun record(send: Send, at: Long): ByteArray {
        val name = send.name.toByteArray(Charsets.UTF_8)
        return ByteBuffer.allocate(256 + name.size).order(ByteOrder.LITTLE_ENDIAN).apply {
            put(LogRecord.VERSION).put(1).putLong(1).putInt(send.uid).putLong(at).putLong(at + 1_000)
            putLong(send.bytes).putLong(0).putLong(send.bytes).putLong(0)
            // TCP, opened, named by its hello (1) or not at all (4), no ECH, no DNS of its own, over and not one that came in.
            put(6).put(0).put((if (name.isEmpty()) 4 else 1).toByte()).put(0).put(0).put(0)
            put(ADDRESS.size.toByte()).put(ADDRESS).putShort(443).putInt(0).put(0)
            put(name.size.toByte()).put(name).put(0).put(0)
            // Its state, directly, through no tunnel and no proxy, and not blocked.
            put(send.state.toByte()).put(0).putInt(0).put(0).put(0)
        }.let { b -> b.array().copyOf(b.position()) }
    }
}
