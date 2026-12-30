package org.visadahyu.datapavan.network.log

import org.visadahyu.datapavan.network.activity.BaselineStore
import org.visadahyu.datapavan.network.activity.PastDays
import org.visadahyu.datapavan.network.summary.NoticeMarks
import org.visadahyu.datapavan.safety.Stores
import org.visadahyu.datapavan.safety.Profile
import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.content.SharedPreferences
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import android.util.Log
import androidx.core.content.edit
import androidx.core.database.sqlite.transaction
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The network part's connection log (W4, ADR 0037): the engine's records, each sealed under a key for its day,
 * in app-private SQLite. A day key lives in memory only while its day is today, and on disk only
 * wrapped by the Keystore key pair, whose private key works only on an unlocked phone. Expiry deletes
 * the days past retention, rows and keys together; the wipe deletes the database and the key pair.
 * Retention 0 writes nothing and keeps nothing.
 *
 * Beside them, under the same day keys, the sensor log's own records ([SensorRecord], ADR 0060 decision 3) and those of the days
 * themselves ([DayRecord], ADR 0061 decision 4), which it asks for before each batch ([beside]); and for each day that is over and
 * was looked back at, what it adds up to ([sums]). Each reader passes over the others' kinds.
 *
 * Expiry does not wait for traffic: it runs when the process makes the log, when the tunnel starts,
 * when the screen opens, before every read, count and write, and from a job about every six hours
 * ([LogExpiryJob]). What lies past retention is never read back, even before expiry has run.
 *
 * Everything runs on one thread of its own, never on the engine's or the screen's, and nothing that
 * fails there reaches the tunnel: each failure is counted ([failures]) and logged without any
 * destination.
 */
class ConnectionLog internal constructor(
    private val context: Context,
    private val name: String,
    private val prefs: SharedPreferences,
    private val wrap: KeyWrap,
    private val clock: LogClock,
    /** Asked to keep the expiry job scheduled (true) or to cancel it (false). */
    private val expiryJob: (Boolean) -> Unit = {},
    /** ADR 0047's switch, which makes the retention 0. */
    private val profileOn: () -> Boolean = { false },
    /** Told that what was read of the days goes from memory: at each wipe, and each time a retention is chosen (ADR 0061, decision 4). */
    private val forgetRead: () -> Unit = {},
) {
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "network-log") }
    private var database: Database? = null

    /** Today's day key in memory, by day: the key's row and the key. Other days' are cleared. */
    private val keys = HashMap<Long, Pair<Long, ByteArray>>()
    private val sealers = HashMap<Long, Sealer>()

    /** The first day kept when expiry last ran ([NOTHING_KEPT] for retention 0), or null: expiry runs again once that moves. */
    private var expiredBefore: Long? = null
    private var jobAsked = false

    /** How many wipes there were: a day looked at before one is none of the log's after it. */
    private var wipes = 0

    /** How often rows went by their age: with the [wipes], what a count that is to be gone on from must not have behind it. */
    private var expiries = 0
    private val failed = AtomicInteger()
    private val skipped = AtomicInteger()

    private val lockFlow = MutableStateFlow(Lock.NO_KEY_YET)

    /** The log's [Lock], kept current as its key pair is made and destroyed, for the screen. */
    val lock: StateFlow<Lock> = lockFlow.asStateFlow()

    init {
        submit(
            guarded {
                tidy()
                lockFlow.value = lockNow()
                if (hasFile && retentionDays > 0) {
                    expiryJob(true)
                    jobAsked = true
                }
            },
        )
    }

    /**
     * Days the log keeps: 0 (none), 1, 7 or 30. With ADR 0047's profile on it is 0 whatever is stored, so that nothing is
     * written, nothing read back and whatever is left goes (W9, part 1, decision 2); turning the profile on stores 0
     * ([storedRetentionDays]), which turning it off leaves as it is.
     */
    var retentionDays: Int
        get() = if (profileOn()) 0 else storedRetentionDays
        set(days) {
            require(days in RETENTION_CHOICES)
            val begins = days > 0 && storedRetentionDays == 0
            prefs.edit { putInt(RETENTION, days) }
            forgetRead()
            worker.execute(
                guarded {
                    // What was in use before the user chose to keep a history is not written into it.
                    if (begins) forgetBeside()
                    tidy(force = true)
                },
            )
        }

    /** The retention as the user chose it, whatever the profile says. */
    val storedRetentionDays: Int get() = prefs.getInt(RETENTION, DEFAULT_RETENTION)

    /**
     * Whether the user chose a retention (W9, part 2; the audit's minor 14), beside the value, so that "none" chosen and
     * "not asked yet" are told apart: onboarding and the checklist ask while it is false. ADR 0047's profile forgets it
     * ([forgetAsked]), so that turning the profile off asks again (decision 4).
     */
    val retentionAsked: Boolean get() = prefs.getBoolean(RETENTION_ASKED, false)

    /** The user's choice of retention, from onboarding, the network screen or the profile's screen: kept, and asked. */
    fun choose(days: Int) {
        retentionDays = days
        prefs.edit { putBoolean(RETENTION_ASKED, true) }
    }

    /** ADR 0047's profile, turned on: the next time it is off, the retention is asked again. */
    fun forgetAsked() {
        if (prefs.contains(RETENTION_ASKED)) prefs.edit { remove(RETENTION_ASKED) }
    }

    /** ADR 0047's wipe (decision 7): the log's settings too, through the preferences, the retention back to none. */
    fun forgetSettings() {
        if (prefs.all.isNotEmpty()) prefs.edit(commit = true) { clear() }
    }

    /** What failed on the log's thread since the process made the log: none means every record offered was kept. */
    val failures: Int get() = failed.get()

    /**
     * Records skipped since the process made the log, written or read: of a version this does not read
     * ([LogRecord.parse]), or malformed. Never a failure of the log itself, and never a crash.
     */
    val skippedRecords: Int get() = skipped.get()

    /**
     * Who else holds rows for the log while the tunnel runs, the sensor log's and the days' marks; null while it does not. Asked on the log's own
     * thread just before each of the engine's batches is written, never by a timer, so that its rows lie among the flows'
     * batches as the flows do.
     */
    @Volatile
    internal var beside: HeldRows? = null

    /** Writes what [held], which has ended, still holds, and asks it for no more. */
    internal fun last(held: HeldRows) {
        if (beside === held) beside = null
        submit(guarded { writeNow(ByteArray(0), pastRetention = false, held) })
    }

    /** Writes a batch of records from the engine (core/net/src/log.rs). */
    fun write(batch: ByteArray) = write(batch, pastRetention = false)

    /** Debug builds: runs inside a batch's transaction before each record's row, so that a test can fail the database there. */
    @Volatile
    internal var beforeRecord: () -> Unit = {}

    /** How many rows of a day one part of [sums] opens: some tenths of a second on an old phone, by an estimate. The log's model test has fewer. */
    @Volatile
    internal var partRows = 2_000

    /** Debug builds: [pastRetention] keeps records that retention has already passed, as if put back by hand. */
    internal fun write(batch: ByteArray, pastRetention: Boolean) {
        submit(guarded { writeNow(batch, pastRetention, beside) })
    }

    /** Deletes what retention no longer keeps; [done] runs on the log's thread afterwards. */
    fun expire(done: () -> Unit = {}) = expireNow(done) {}

    /**
     * What [LogExpiryJob] does every six hours or so: [expire], and what the sensor log has due written, since with no traffic
     * there is no batch of the engine's for it to go with.
     */
    internal fun expireAndWrite(done: () -> Unit) = expireNow(done) { writeHeld(beside, pastRetention = false) }

    private fun expireNow(done: () -> Unit, then: () -> Unit) {
        submit(
            guarded {
                try {
                    tidy()
                    then()
                } finally {
                    done()
                }
            },
        )
    }

    /** Deletes the database and the key pair; [done] runs on the log's thread with whether nothing is left. */
    fun wipe(done: (Boolean) -> Unit = {}) {
        submit(
            guarded {
                var gone = false
                try {
                    gone = wipeNow()
                } finally {
                    done(gone)
                }
            },
        )
    }

    /** Waits until everything given to the log so far is done, at most [seconds]. */
    fun settle(seconds: Long = 10) {
        onWorker(Unit, seconds) {}
    }

    /** What the log holds, without any destination. */
    data class Counts(val days: Int, val records: Int, val keys: Int)

    /** What the log holds once expiry has run. */
    fun counts(): Counts = onWorker(Counts(0, 0, 0)) {
        tidyOrCount()
        val (records, keys) = storedNow()
        Counts(records.size, records.values.sum(), keys.values.sum())
    }

    /**
     * How many of the days that the log holds a retention of [days] does not keep, for the screen to say before it is chosen ([RetentionTaps]): [told] on
     * the log's thread, with null where the log could not be read.
     */
    internal fun lostBy(days: Int, told: (Int?) -> Unit) = submit(
        guarded {
            tidyOrCount()
            told(
                try {
                    lost(storedNow().first.keys, days, today())
                } catch (e: Exception) {
                    failure("The log's days were not counted", e)
                    null
                },
            )
        },
    )

    /** Debug builds: rows and key rows by day, as the file holds them now, without running expiry first. */
    internal fun stored(): Pair<Map<Long, Int>, Map<Long, Int>> = onWorker(emptyMap<Long, Int>() to emptyMap()) { storedNow() }

    /** Whether the log's key pair exists: not before the first record, nor after a wipe. */
    val hasKey: Boolean get() = wrap.exists()

    /** How the log keeps earlier days shut, as far as its key pair goes (ADR 0037). */
    enum class Lock {
        /** No key pair yet: nothing has been written since the log began or was wiped. */
        NO_KEY_YET,

        /** The key pair works only while the phone is unlocked (on a phone with no screen lock, always). */
        UNLOCKED_ONLY,

        /** The phone refused a key pair tied to its lock, so the log's works at any time. */
        ANY_TIME,
    }

    /** The log's [Lock] now, asked of the Keystore from the calling thread. */
    fun lockNow(): Lock = when {
        !wrap.exists() -> Lock.NO_KEY_YET
        (wrap as? KeystoreWrap)?.unlockedOnly != false -> Lock.UNLOCKED_ONLY
        else -> Lock.ANY_TIME
    }

    /** Whether the database file exists. */
    internal val hasFile: Boolean get() = context.getDatabasePath(name).exists() // Stores: LOG_DB

    /**
     * The records of [day] (days since 1970, local), or null when the day cannot be opened now: a locked
     * phone, or a failure. A day past retention has no records, whatever the file still holds.
     */
    fun read(day: Long): List<LogRecord>? = onWorker(null, 30) { readNow(day, Kind.FLOWS, LogRecord::parse) }

    /**
     * The engine's records of [day] of the app [uid] alone, or null as [read]: its rows are found by its token, and no other app's is opened, so
     * that a look through every day the log keeps holds its thread, on which the engine's records are written, for a moment each time.
     */
    internal fun readOf(day: Long, uid: Int): List<LogRecord>? = onWorker(null, 30) { ofAppNow(day, uid) }

    /** The sensor log's records of [day], as [read] gives the engine's. */
    internal fun sensors(day: Long): List<SensorRecord>? = onWorker(null, 30) { readNow(day, Kind.SENSORS, SensorRecord::parse) }

    /**
     * What [day] adds up to, or null when it cannot be opened now. For a day that is over, the row that holds it is read, one use of
     * the Keystore's key and one row, where there is one that was made by the same [lists] and nothing was written into the day since;
     * else the day's records are counted ([counting]), and the row is kept beside them under the day's last key. A day of many
     * records is read [partRows] at a time, so that the log's writes and other reads go between, and counted on the calling thread.
     *
     * A record that comes late has a new key ([insert]), so a row not under the day's last key is known to be too old by that alone.
     *
     * What lies under a key that never opens again, its key pair gone ([LogKeys]), is passed over, and the day has no hour then: it counts
     * for nothing, and one of which nothing opens is as one that was not kept. Else that one day would close all the others until it goes.
     *
     * [met] takes the key of the day's sums, for [keepKeys]. With [soFar], what an earlier look at the day counted is gone on from, where it still
     * stands, and only what was written since is opened: "Now" asks for today each minute.
     */
    internal fun sums(day: Long, lists: String, met: SumsKeys.Met? = null, soFar: SoFar? = null, counting: () -> DayCount): DayRecord.Sums? {
        val look = onWorker(null, 30) { lookNow(day, lists)?.also { met(met, it) } } ?: return null
        look.sums?.let { return it }
        val count = counting()
        soFar?.let { goOn(look, lists, count, it) }
        while (look.after < look.last) {
            val part = onWorker(null, 30) { partNow(look) } ?: return null
            count.take(part.mapNotNull { bytes -> LogRecord.parse(bytes).also { if (it == null) skipped.incrementAndGet() } })
        }
        val made = DayRecord.Sums(lists, if (look.lost.isEmpty()) look.own.count { it == DayRecord.Hour } else 0, look.own.filterIsInstance<DayRecord.Returned>().flatMapTo(sortedSetOf()) { it.uids }, count.apps())
        val kept = onWorker(null, 30) { made.takeIf { keepNow(look, it) } }
        // A key that never opens again is asked anew each time, and closes the day's hours: such a day is counted whole.
        if (kept != null && look.lost.isEmpty()) soFar?.of(look.day, lists, look.gone, look.last, look.sealers.keys.toSet(), count.counted(), look.own, look.older)
        return kept
    }

    /**
     * Has [look] and [count] go on from [soFar], where that is the same day of the same log by the same [lists], and [count] can take it over. A row's
     * number is higher than those of all rows before it, as long as none went but sums, which are no records: after a wipe or an expiry all is counted
     * anew. So it is where a key of the records counted does not open now: what is not opened anew says no more than they would, on a locked phone too.
     * Whatever [soFar] held goes from it, so that a look that fails on its way leaves nothing that was counted in part.
     */
    private fun goOn(look: Look, lists: String, count: DayCount, soFar: SoFar) {
        val counted = soFar.counted
        val same = soFar.day == look.day && soFar.lists == lists && soFar.gone == look.gone && soFar.last in look.after..look.last
        val open = counted != null && same && onWorker(false, 30) { soFar.keys.all { sealerOf(look, it) != null } }
        if (open && count.goOn(counted)) {
            look.after = soFar.last
            look.own += soFar.own
            look.older += soFar.older
        }
        soFar.forget()
    }

    /**
     * The sums that are kept of the days that are over, made by the same [lists], all by one use of the Keystore's key; none where that key
     * does not open now, and without those whose key was not kept yet: they are read one by one ([sums]). [met] takes the keys.
     */
    internal fun keptSums(lists: String, met: SumsKeys.Met): Map<Long, DayRecord.Sums> = onWorker(emptyMap(), 30) { keptNow(lists, met) }

    /**
     * Keeps the keys of the sums that a reading of every day [met], where one of them was not kept yet, and forgets them. It is all of them anew,
     * under a new key of the past, so that a key of the past that someone came to know opens no day that joins later.
     */
    internal fun keepKeys(met: SumsKeys.Met) = onWorker(Unit, 30) { keepKeysNow(met) }

    /** Today, as days since 1970, in the phone's time zone now. */
    fun today(): Long = dayOf(clock.now())

    /** The local day of a moment, as days since 1970. */
    fun dayOf(millis: Long): Long = clock.dayOf(millis)

    /**
     * Debug builds: runs [sql] on the log's own connection, which pragmas such as max_page_count need,
     * and gives the first column of its first row (-1 for none). It makes the file if there is none.
     */
    internal fun onConnection(sql: String): Long = onWorker(-1L) {
        open().writableDatabase.rawQuery(sql, null).use { if (it.moveToFirst() && it.columnCount > 0) it.getLong(0) else -1L }
    }

    /** Debug builds: finishes what is queued, then closes the database and clears the keys from memory. */
    internal fun close() {
        submit(guarded { forgetKeys { true } })
        worker.shutdown()
        worker.awaitTermination(30, TimeUnit.SECONDS)
        database?.close()
        database = null
    }

    /** A look at a day for [sums]: what it adds up to, where that is known already; else what its parts are read by. */
    private class Look(val day: Long, val wrapped: Map<Long, ByteArray>, val wipes: Int, val gone: Int) {
        /** The day's keys, unwrapped once each while it is read, and those that never open again. */
        val sealers = HashMap<Long, Sealer>()
        val lost = HashSet<Long>()

        /** The last of them, under which the sums are kept. */
        val lastKey: Long = wrapped.keys.maxOrNull() ?: 0
        var sums: DayRecord.Sums? = null

        /** The rows still to be read: those behind the one, up to the other. */
        var after = 0L
        var last = 0L

        /** What was met of the day's own rows, and which of them are sums that others take the place of. */
        val own = ArrayList<DayRecord>()
        val older = ArrayList<Long>()
    }

    private fun lookNow(day: Long, lists: String): Look? {
        tidyOrCount()
        val db = if (retentionDays == 0 || day < firstKept()) null else existing()?.readableDatabase
        val wrapped = db?.rawQuery("SELECT id, wrapped FROM day_keys WHERE day = $day", null)?.use {
            buildMap { while (it.moveToNext()) put(it.getLong(0), it.getBlob(1)) }
        }
        val look = Look(day, wrapped.orEmpty(), wipes, wipes + expiries)
        // A key with no records is what a batch that failed left.
        val any = db?.rawQuery("SELECT 1 FROM records WHERE day = $day LIMIT 1", null)?.use { it.moveToFirst() }
        if (db == null || any != true) return look.also { it.sums = DayRecord.Sums(lists, 0, emptySet(), emptyMap()) }
        val sealer = sealerOf(look, look.lastKey)
        if (sealer == null) {
            if (!neverOpens(look, look.lastKey)) return null
        } else {
            look.sums = sumsUnder(db, day, sealer.ofSums, lists)
        }
        rowsOf(db, day)?.let { (first, last) ->
            look.after = first - 1
            look.last = last
        }
        return look
    }

    /** The sums of [day] that [sealer] opens, the one of its sums, or null where there are none or other lists than [lists] made them. */
    private fun sumsUnder(db: SQLiteDatabase, day: Long, sealer: Sealer, lists: String): DayRecord.Sums? {
        val token = sealer.token(Sealer.SUMS)
        return db.rawQuery("SELECT sealed FROM records WHERE day = $day AND app = x'${token.joinToString("") { "%02x".format(it) }}'", null).use {
            var sums: DayRecord.Sums? = null
            while (it.moveToNext()) {
                val kept = sealer.open(it.getBlob(0), token)?.let(DayRecord::parse) as? DayRecord.Sums
                if (kept?.lists == lists) sums = kept
            }
            sums
        }
    }

    /** Gives [met] the key of the sums of a day that is over, as the day's own key has just opened it. */
    private fun met(met: SumsKeys.Met?, look: Look) {
        if (met == null || look.day >= today()) return
        if (met.wipes == null) met.wipes = look.wipes
        look.sealers[look.lastKey]?.let { met.add(look.lastKey, it.sumsKey(), kept = false) }
    }

    /** The last key of a day that is over, under which its sums are kept: which day, and the key as its row has it. */
    private class LastKey(val day: Long, val wrapped: ByteArray)

    private fun lastKeys(db: SQLiteDatabase): Map<Long, LastKey> = db.rawQuery(
        "SELECT id, day, wrapped FROM day_keys WHERE day >= ${firstKept()} AND day < ${today()} AND id IN (SELECT MAX(id) FROM day_keys GROUP BY day)", null,
    ).use {
        buildMap { while (it.moveToNext()) put(it.getLong(0), LastKey(it.getLong(1), it.getBlob(2))) }
    }

    /** [keptSums], in one go: the past's key is in memory for this long and no longer. Whatever fails here, each day's own key is there. */
    private fun keptNow(lists: String, met: SumsKeys.Met): Map<Long, DayRecord.Sums> {
        tidyOrCount()
        met.wipes = wipes
        val db = (if (retentionDays == 0) null else existing())?.readableDatabase ?: return emptyMap()
        var past: ByteArray? = null
        try {
            if (!hasPast(db)) return emptyMap()
            val wrapped = db.rawQuery("SELECT wrapped FROM past_key", null).use { if (it.moveToFirst()) it.getBlob(0) else null } ?: return emptyMap()
            val key = wrap.unwrap(wrapped)?.also { past = it }?.takeIf { it.size == Sealer.KEY } ?: return emptyMap()
            val sealed = db.rawQuery("SELECT key, sealed FROM past_days", null).use {
                buildMap { while (it.moveToNext()) put(it.getLong(0), it.getBlob(1)) }
            }
            return buildMap {
                for ((id, of) in lastKeys(db)) {
                    val sums = sealed[id]?.let { SumsKeys.open(key, it, id, of.day, of.wrapped) } ?: continue
                    met.add(id, sums, kept = true)
                    sumsUnder(db, of.day, Sealer(sums, of.day, id), lists)?.let { put(of.day, it) }
                }
            }
        } catch (e: Exception) {
            failure("The days' kept sums were not read at once", e)
            return emptyMap()
        } finally {
            past?.fill(0)
        }
    }

    /**
     * [keepKeys]. The tables are made here, in the same transaction, and not as the database is opened: on a full disk that would keep the
     * log from being written, read and expired, where here it costs what they are for.
     */
    private fun keepKeysNow(met: SumsKeys.Met) {
        val past = Sealer.newDayKey()
        try {
            tidyOrCount()
            val db = (if (!met.anew || met.wipes != wipes || retentionDays == 0) null else existing())?.writableDatabase ?: return
            val last = lastKeys(db).filterKeys(met.keys::containsKey)
            if (last.isEmpty()) return
            val wrapped = wrap.wrap(past)
            db.transaction {
                execSQL("CREATE TABLE IF NOT EXISTS past_key (id INTEGER PRIMARY KEY, wrapped BLOB NOT NULL)")
                execSQL("CREATE TABLE IF NOT EXISTS past_days (key INTEGER PRIMARY KEY REFERENCES day_keys(id) ON DELETE CASCADE, sealed BLOB NOT NULL)")
                delete("past_days", null, null)
                delete("past_key", null, null)
                beforeRecord()
                insertOrThrow("past_key", null, ContentValues().apply { put("wrapped", wrapped) })
                for ((id, of) in last) {
                    val sealed = SumsKeys.seal(past, met.keys.getValue(id), id, of.day, of.wrapped)
                    insertOrThrow("past_days", null, ContentValues().apply { put("key", id); put("sealed", sealed) })
                }
            }
        } catch (e: Exception) {
            failure("The keys of the days' sums were not kept", e)
        } finally {
            past.fill(0)
            met.forget()
        }
    }

    /** Whether the tables of [keepKeysNow] were made. */
    private fun hasPast(db: SQLiteDatabase): Boolean =
        db.rawQuery("SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name IN ('past_key', 'past_days')", null).use { it.moveToFirst() && it.getInt(0) == 2 }

    /** The first and the last row of [day], or null for a day that has none. */
    private fun rowsOf(db: SQLiteDatabase, day: Long): Pair<Long, Long>? = db.rawQuery("SELECT MIN(id), MAX(id) FROM records WHERE day = $day", null).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) to it.getLong(1) else null
    }

    /** The sealer of the key [id] of the day looked at, or null where it cannot be opened now. */
    private fun sealerOf(look: Look, id: Long): Sealer? = look.sealers[id] ?: (
        sealers[look.day]?.takeIf { keys[look.day]?.first == id } ?: look.wrapped[id]?.let(wrap::unwrap)?.let { key -> Sealer(key, look.day, id).also { key.fill(0) } }
        )?.also { look.sealers[id] = it }

    /**
     * Whether the key [id] of the day looked at, which did not open, never will: the key pair opens what it wraps now, and this one not, twice
     * over, since a Keystore that is busy can refuse a good one now and then.
     */
    private fun neverOpens(look: Look, id: Long): Boolean =
        id in look.lost || (0 until 2).all { wrap.opens() && look.wrapped[id]?.let(wrap::unwrap)?.also { it.fill(0) } == null }.also { if (it) look.lost += id }

    /**
     * The engine's next records of the day looked at, opened, or null where a key cannot be opened now or a wipe came between. In the
     * order of the rows, which is that of the table: `+day` keeps SQLite from the index, by which every part would sort the whole day anew.
     */
    private fun partNow(look: Look): List<ByteArray>? {
        if (look.wipes != wipes) return null
        val db = existing()?.readableDatabase
        val records = ArrayList<ByteArray>()
        var rows = 0
        db?.rawQuery(
            "SELECT id, key, app, sealed FROM records WHERE id > ${look.after} AND id <= ${look.last} AND +day = ${look.day} ORDER BY id LIMIT $partRows", null,
        )?.use {
            while (it.moveToNext()) {
                rows++
                look.after = it.getLong(0)
                val sealer = sealerOf(look, it.getLong(1)) ?: if (neverOpens(look, it.getLong(1))) continue else return null
                val opened = openRow(sealer, it.getBlob(3), it.getBlob(2))
                if (opened == null) failure("A record did not open") else when (kindOf(opened)) {
                    Kind.FLOWS -> records += opened
                    Kind.SENSORS -> Unit
                    Kind.DAYS -> {
                        val own = DayRecord.parse(opened)
                        if (own == null) skipped.incrementAndGet() else look.own += own
                        if (own is DayRecord.Sums) look.older += look.after
                    }
                }
            }
        }
        if (rows < partRows) look.after = look.last
        return records
    }

    /**
     * Keeps [sums] beside the records they were made from, in the place of older ones, where the day is over and nothing was written
     * into it since the look; a failure is counted, and the sums are read all the same. False where the day is gone by now, by a wipe or
     * its age.
     */
    private fun keepNow(look: Look, sums: DayRecord.Sums): Boolean {
        tidyOrCount()
        val db = existing()?.writableDatabase
        if (db == null || look.wipes != wipes || retentionDays == 0 || look.day < firstKept()) return false
        val key = db.rawQuery("SELECT MAX(id) FROM day_keys WHERE day = ${look.day}", null).use { if (it.moveToFirst()) it.getLong(0) else 0 }
        if (look.day >= today() || key != look.lastKey || rowsOf(db, look.day)?.second != look.last) return true
        val sealer = sealerOf(look, key) ?: return true
        val bytes = sums.bytes()
        if (bytes.size > MOST_SUMS) return true
        try {
            db.transaction {
                for (id in look.older) delete("records", "id = $id", null)
                insertRow(this, look.day, sealer.ofSums, sealer.sumsToken, bytes)
            }
        } catch (e: Exception) {
            failure("A day's sums were not kept", e)
        }
        return true
    }

    /** A row that [sealer]'s key sealed: the day's sums by the key of their own, told by their token. */
    private fun openRow(sealer: Sealer, sealed: ByteArray, token: ByteArray): ByteArray? =
        (if (token.contentEquals(sealer.sumsToken)) sealer.ofSums else sealer).open(sealed, token)

    /** Which of the log's three kinds of row a record is, by its first byte. */
    private enum class Kind { FLOWS, SENSORS, DAYS }

    private fun kindOf(record: ByteArray): Kind = when {
        SensorRecord.isOne(record) -> Kind.SENSORS
        DayRecord.isOne(record) -> Kind.DAYS
        else -> Kind.FLOWS
    }

    private fun ofAppNow(day: Long, uid: Int): List<LogRecord>? {
        tidyOrCount()
        if (retentionDays == 0 || day < firstKept()) return emptyList()
        val db = existing()?.readableDatabase ?: return emptyList()
        // A key with no records is what a batch that failed left: it closes nothing.
        val keysOfDay = db.rawQuery(
            "SELECT id, wrapped FROM day_keys k WHERE day = $day AND EXISTS (SELECT 1 FROM records r WHERE r.day = $day AND r.key = k.id) ORDER BY id", null,
        ).use {
            buildList { while (it.moveToNext()) add(it.getLong(0) to it.getBlob(1)) }
        }
        val records = mutableListOf<LogRecord>()
        for ((id, wrapped) in keysOfDay) {
            val sealer = sealers[day]?.takeIf { keys[day]?.first == id } ?: wrap.unwrap(wrapped)?.let { key -> Sealer(key, day, id).also { key.fill(0) } } ?: return null
            val token = sealer.token(uid)
            db.rawQuery("SELECT sealed FROM records WHERE day = $day AND app = x'${token.joinToString("") { "%02x".format(it) }}' AND key = $id ORDER BY id", null).use {
                while (it.moveToNext()) {
                    val opened = sealer.open(it.getBlob(0), token)
                    if (opened != null && kindOf(opened) != Kind.FLOWS) continue
                    val record = opened?.let(LogRecord::parse)
                    when {
                        opened == null -> failure("A record did not open")
                        record == null -> skipped.incrementAndGet()
                        else -> records += record
                    }
                }
            }
        }
        return records
    }

    /** The records of [day] of one [kind], by [parse]; the others' are passed over. */
    private fun <T : Any> readNow(day: Long, kind: Kind, parse: (ByteArray) -> T?): List<T>? {
        tidyOrCount()
        if (retentionDays == 0 || day < firstKept()) return emptyList()
        val db = existing() ?: return emptyList()
        val records = mutableListOf<T>()
        val rows = db.readableDatabase.rawQuery(
            "SELECT k.id, k.wrapped, r.app, r.sealed FROM records r JOIN day_keys k ON r.key = k.id WHERE r.day = ? ORDER BY r.id",
            arrayOf(day.toString()),
        )
        rows.use {
            val opened = HashMap<Long, Sealer?>()
            while (it.moveToNext()) {
                val keyId = it.getLong(0)
                val sealer = opened.getOrPut(keyId) {
                    sealers[day]?.takeIf { keys[day]?.first == keyId } ?: wrap.unwrap(it.getBlob(1))?.let { key ->
                        Sealer(key, day, keyId).also { key.fill(0) }
                    }
                } ?: return null
                val opened = openRow(sealer, it.getBlob(3), it.getBlob(2))
                if (opened != null && kindOf(opened) != kind) continue
                val record = opened?.let(parse)
                when {
                    opened == null -> failure("A record did not open")
                    record == null -> skipped.incrementAndGet()
                    else -> records += record
                }
            }
        }
        return records
    }

    /**
     * Writes [batch], and after it, on their own, the rows held [beside]: these may need the key of a day that is over, and a
     * Keystore or a disk that fails then takes no flow with it.
     */
    private fun writeNow(batch: ByteArray, pastRetention: Boolean, beside: HeldRows?) {
        tidyOrCount()
        if (retentionDays > 0) insert(file(batch, clock, firstKept(), pastRetention) { skipped.incrementAndGet() })
        writeHeld(beside, pastRetention)
    }

    /**
     * Writes the rows [beside] has due, together or not at all: those not written stay held, and come with the next batch. With
     * retention 0, and for days past it, they are dropped; and with a retention of a day every day's record is, the one of a
     * tunnel that stops within its day too, so that what the choice says of it is true (ADR 0060, decision 3). What serves the
     * comparison of days alone is dropped with any retention under [KEPT_TO_COMPARE].
     */
    private fun writeHeld(beside: HeldRows?, pastRetention: Boolean) {
        val held = beside?.due() ?: return
        val kept = held.filter {
            (pastRetention || it.day >= firstKept()) && (retentionDays > 1 || !it.ofWholeDay) && (retentionDays >= KEPT_TO_COMPARE || !it.forComparing)
        }
        if (retentionDays > 0) insert(kept.map { Filed(null, it.bytes, it.day) })
        beside.written()
    }

    private fun insert(records: List<Filed>) {
        if (records.isEmpty()) return
        val db = open().writableDatabase
        // Each new day key's row is committed on its own before the batch: a batch that fails then
        // leaves no key in memory whose row the database does not have. A key row with no records is
        // harmless and goes with its day.
        val byDay = records.map { it.day }.distinct().associateWith { sealerFor(db, it) }
        db.transaction {
            for (record in records) {
                val day = record.day
                val sealer = byDay.getValue(day)
                insertRow(this, day, sealer, sealer.token(record.record?.uid), record.bytes)
            }
        }
        // A late record of an earlier day drew a key of its own; it does not stay in memory.
        forgetKeys { it != today() }
        if (!jobAsked) {
            expiryJob(true)
            jobAsked = true
        }
    }

    private fun insertRow(db: SQLiteDatabase, day: Long, sealer: Sealer, token: ByteArray, bytes: ByteArray) {
        beforeRecord()
        db.insertOrThrow(
            "records", null,
            ContentValues().apply {
                put("day", day)
                put("key", sealer.keyId)
                put("app", token)
                put("sealed", sealer.seal(bytes, token))
            },
        )
    }

    /** The key for [day]: the one in memory, else a fresh one, stored only wrapped, its row committed. */
    private fun sealerFor(db: SQLiteDatabase, day: Long): Sealer {
        sealers[day]?.let { return it }
        val key = Sealer.newDayKey()
        try {
            val id = db.insertOrThrow("day_keys", null, ContentValues().apply { put("day", day); put("wrapped", wrap.wrap(key)) })
            // The first day key also made the key pair.
            if (lockFlow.value == Lock.NO_KEY_YET) lockFlow.value = lockNow()
            keys[day] = id to key
            return Sealer(key, day, id).also { sealers[day] = it }
        } catch (e: Exception) {
            key.fill(0)
            throw e
        }
    }

    /**
     * Clears every day key but today's from memory (best effort: the JVM may keep copies), and deletes
     * the days past retention, rows and keys together, once the first day kept has moved (or [force]).
     * With retention 0 nothing is kept: whatever is left goes, as by the wipe.
     */
    private fun tidy(force: Boolean = false) {
        val today = today()
        forgetKeys { it != today }
        if (retentionDays == 0) {
            if (!force && expiredBefore == NOTHING_KEPT) return
            if ((hasFile || wrap.exists()) && !wipeNow()) return
            expiredBefore = NOTHING_KEPT
            return
        }
        val first = firstKept()
        if (!force && expiredBefore == first) return
        var went = 0
        existing()?.writableDatabase?.transaction {
            went = delete("records", "day < ?", arrayOf(first.toString()))
            delete("day_keys", "day < ?", arrayOf(first.toString()))
        }
        // The numbers of rows that went are given again, where they were the last.
        if (went > 0) expiries++
        expiredBefore = first
    }

    /**
     * [tidy] before a read, a count or a write, which go on if it fails: what lies past retention is
     * still never read back nor written, and expiry runs again at the next moment.
     */
    private fun tidyOrCount() {
        try {
            tidy()
        } catch (e: Exception) {
            failure("Expiry failed", e)
        }
    }

    private fun firstKept(): Long = today() - retentionDays + 1

    private fun forgetKeys(which: (Long) -> Boolean) {
        for (day in keys.keys.filter(which)) {
            keys.remove(day)?.second?.fill(0)
            sealers.remove(day)
        }
    }

    /** Has [beside] forget what waits; its failure stops neither a wipe nor a choice. */
    private fun forgetBeside() {
        try {
            beside?.forget()
        } catch (e: Exception) {
            failure("What waited beside the log was not forgotten", e)
        }
    }

    /** Whether nothing is left: no file and no key pair. What waits to be written goes first, whatever becomes of the file. */
    private fun wipeNow(): Boolean {
        wipes++
        forgetRead()
        forgetBeside()
        forgetKeys { true }
        database?.close()
        database = null
        context.deleteDatabase(name) // Stores: LOG_DB
        expiredBefore = null
        wrap.destroy()
        lockFlow.value = lockNow()
        val gone = !hasFile && !wrap.exists()
        if (!gone) failure("The wipe left something")
        if (retentionDays == 0) {
            if (gone) {
                expiryJob(false)
                jobAsked = false
            } else if (!jobAsked) {
                // What the Keystore or the disk would not let go of is tried again by the expiry job, rather than left
                // until the process starts again (the model's seed 3273579274, 2026-12-02).
                expiryJob(true)
                jobAsked = true
            }
        }
        return gone
    }

    private fun storedNow(): Pair<Map<Long, Int>, Map<Long, Int>> {
        val db = existing() ?: return emptyMap<Long, Int>() to emptyMap()
        fun byDay(table: String) = db.readableDatabase.rawQuery("SELECT day, COUNT(*) FROM $table GROUP BY day", null).use {
            buildMap { while (it.moveToNext()) put(it.getLong(0), it.getInt(1)) }
        }
        return byDay("records") to byDay("day_keys")
    }

    private fun open(): Database = database ?: Database(context, name).also { database = it }

    private fun existing(): Database? = database ?: if (hasFile) open() else null

    /** A task that counts its failure instead of ending the process, and the tunnel with it. */
    private fun guarded(task: () -> Unit) = Runnable {
        try {
            task()
        } catch (e: Exception) {
            failure("A task failed", e)
        }
    }

    private fun submit(task: Runnable) {
        try {
            worker.execute(task)
        } catch (e: RejectedExecutionException) {
            failure("The log is closed", e)
        }
    }

    /** Runs [task] on the log's thread and waits for its answer, or gives [fallback] if it fails. */
    private fun <T> onWorker(fallback: T, seconds: Long = 10, task: () -> T): T = try {
        worker.submit<T> {
            try {
                task()
            } catch (e: Exception) {
                failure("A task failed", e)
                fallback
            }
        }.get(seconds, TimeUnit.SECONDS)
    } catch (e: TimeoutException) {
        failure("A task did not finish in time", e)
        fallback
    } catch (e: ExecutionException) {
        failure("A task failed", e)
        fallback
    } catch (e: RejectedExecutionException) {
        failure("The log is closed", e)
        fallback
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        fallback
    }

    private fun failure(what: String, e: Exception? = null) {
        failed.incrementAndGet()
        // Only what failed and the kind of error: an error's message could quote what was being written.
        Log.w(TAG, if (e == null) what else "$what: ${e.javaClass.name}")
    }

    private class Database(context: Context, name: String) : SQLiteOpenHelper(context, name, null, 1) { // Stores: LOG_DB
        override fun onConfigure(db: SQLiteDatabase) {
            // Deleted rows' pages are overwritten in the file; what flash memory keeps is sealed anyway.
            // A pragma that answers with a row: Android's execSQL refuses it.
            db.rawQuery("PRAGMA secure_delete = ON", null).use { it.moveToFirst() }
            db.setForeignKeyConstraintsEnabled(true)
        }

        override fun onCreate(db: SQLiteDatabase) {
            db.execSQL("CREATE TABLE day_keys (id INTEGER PRIMARY KEY, day INTEGER NOT NULL, wrapped BLOB NOT NULL)")
            db.execSQL(
                "CREATE TABLE records (id INTEGER PRIMARY KEY, day INTEGER NOT NULL, " +
                    "key INTEGER NOT NULL REFERENCES day_keys(id), app BLOB NOT NULL, sealed BLOB NOT NULL)",
            )
            db.execSQL("CREATE INDEX records_by_day_and_app ON records (day, app)")
        }

        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
    }

    /** A row to write: its bytes, the day it is filed under, and the engine's record; null for one held [beside]. */
    internal class Filed(val record: LogRecord?, val bytes: ByteArray, val day: Long)

    companion object {
        private const val TAG = "NetworkLog"
        private val NAME = Stores.LOG_DB.name
        private val PREFS = Stores.LOG_PREFS.name
        private const val RETENTION = "retention_days"
        private const val RETENTION_ASKED = "retention_asked"
        // No log becomes evidence by default (ADR 0040): it keeps nothing until the user chooses, at
        // onboarding once W9 brings it, and in the log's settings until then.
        private const val DEFAULT_RETENTION = 0
        private const val NOTHING_KEPT = Long.MIN_VALUE
        val RETENTION_CHOICES = listOf(0, 1, 7, 30)

        /** How many of the [stored] days (since 1970, local) a retention of [days] does not keep, where [today] is the last: with none, every one. */
        internal fun lost(stored: Collection<Long>, days: Int, today: Long): Int = if (days == 0) stored.size else stored.count { it <= today - days }

        /** How many days the log must keep for an app's days to be compared (ADR 0061, decision 4). */
        const val KEPT_TO_COMPARE = 30

        /** The longest sums that are kept, well below what Android hands over of one row (2 MB): some three thousand apps with every number. */
        private const val MOST_SUMS = 1_000_000

        // Holds only the application's context, which lives as long as the process.
        @SuppressLint("StaticFieldLeak")
        @Volatile
        private var instance: ConnectionLog? = null

        /**
         * The records of [batch] that the log keeps, each with the day it is filed under: the local day of
         * its start, in the zone [clock] gives, read once for the batch, so that a zone that changes while
         * the batch is written, as on a journey or when the user sets it, cannot file one record under a day
         * whose key the batch did not draw (review 1 of W5's first part, names, finding 6). Days before
         * [first] are left out unless [pastRetention]; [skipped] is called for each record not read.
         */
        internal fun file(
            batch: ByteArray,
            clock: LogClock,
            first: Long,
            pastRetention: Boolean,
            skipped: () -> Unit,
        ): List<Filed> {
            val zone = clock.zone()
            return LogRecord.batch(batch, skipped)
                .map { (record, bytes) -> Filed(record, bytes, clock.dayOf(record.start, zone)) }
                .filter { pastRetention || it.day >= first }
        }

        /** What was read of the days goes from memory, and where no baseline tells them, what the opt-in notice knows of their marks. */
        private fun forgetDays(context: Context) {
            PastDays.current.forget()
            if (!BaselineStore.of(context).on) NoticeMarks.of(context).forget()
        }

        /** The process's one log. */
        fun of(context: Context): ConnectionLog = instance ?: synchronized(this) {
            instance ?: run {
                val app = context.applicationContext
                val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE) // Stores: LOG_PREFS
                ConnectionLog(app, NAME, prefs, KeystoreWrap(prefs, Stores.LOG_KEY.name, screenLockOf(app)), LogClock.Phone, { keep -> LogExpiryJob.keep(app, keep) }, { Profile.on(app) }, { forgetDays(app) })
                    .also { instance = it }
            }
        }
    }
}

/** Counts the records of one day for its sums ([ConnectionLog.sums]), told them a part at a time in the order they were written. */
internal interface DayCount {
    fun take(records: List<LogRecord>)

    /** Each app's day, once every record was taken. */
    fun apps(): Map<Int?, DayRecord.App>

    /** What was counted, for another count to go on from ([goOn]): numbers alone, no name of a host, and nothing of whoever asked. */
    fun counted(): Counted

    /** Takes over what an earlier count of the same day [counted]; false where that does not hold any more, and all is to be counted anew. */
    fun goOn(counted: Counted): Boolean

    /** What one count hands to the next, which knows its form. */
    interface Counted
}

/**
 * How far a day was counted, for the next look at it ([ConnectionLog.sums]): its numbers and the last row they hold, and no key. It is what was read
 * of a day, so it stays no longer than that ([org.visadahyu.datapavan.network.activity.PastDays]), and one look at a time has it.
 */
internal class SoFar {
    var day = Long.MIN_VALUE
        private set
    var lists = ""
        private set

    /** How often rows had gone from the log, by a wipe or by their age. */
    var gone = 0
        private set

    /** The last row that was counted. */
    var last = 0L
        private set

    /** The rows of the keys that sealed what was counted: which they are, and nothing that opens anything. */
    var keys: Set<Long> = emptySet()
        private set

    /** Null while nothing is held. */
    var counted: DayCount.Counted? = null
        private set

    /** What was met of the day's own rows, and which of them are sums that others take the place of. */
    var own: List<DayRecord> = emptyList()
        private set
    var older: List<Long> = emptyList()
        private set

    fun of(day: Long, lists: String, gone: Int, last: Long, keys: Set<Long>, counted: DayCount.Counted, own: List<DayRecord>, older: List<Long>) {
        this.day = day
        this.lists = lists
        this.gone = gone
        this.last = last
        this.keys = keys
        this.counted = counted
        // Sums are passed over by a count, and are the largest rows there are.
        this.own = own.filter { it !is DayRecord.Sums }
        this.older = older.toList()
    }

    fun forget() {
        counted = null
        keys = emptySet()
        own = emptyList()
        older = emptyList()
    }
}
